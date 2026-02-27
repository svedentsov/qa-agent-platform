import React, { FC, useEffect, useState, useCallback, useRef } from 'react';
import { UploadCloud, Plus, FileText, Upload } from 'lucide-react';
import * as ReactDOM from 'react-dom';
import { useThemeStore } from '../../../state/useThemeStore';
import { useFileManagerStore } from '../hooks/useFileManagerStore';
import { useFileUpload } from '../hooks/useFileUpload';
import { useKnowledgeBase } from '../hooks/useKnowledgeBase';
import { useDragAndDrop } from '../../../hooks/useDragAndDrop';
import { SearchInput, SectionHeader, Heading } from '../../../components';
import { KnowledgeConfigPanel } from '../components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../components/FileUploadProgress';
import { PaginationControls } from '../components/PaginationControls';
import { FileViewerModal } from '../components/FileViewerModal';
import { ItemEditor } from '../components/ItemEditor';
import { FilterBar } from '../components/FilterBar';
import { DataGrid } from '../components/DataGrid';
import { GenerateTestsModal } from '../components/GenerateTestsModal';
import { LinkToProjectModal } from '../components/LinkToProjectModal';
import { StatsFooter } from '../components/StatsFooter';
import { CollectionListSidebar } from '../components/CollectionListSidebar';
import { CollectionPanel } from '../components/CollectionPanel';
import { KnowledgeCoverageDashboard } from '../components/KnowledgeCoverageDashboard';
import { BarChart3 } from 'lucide-react';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import { FileDto } from '../../../types';
import { KnowledgeCollection } from '../types/collection.types';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeBasePage.module.css';

export const KnowledgeBasePage: FC = () => {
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
    const [isCreateMenuOpen, setIsCreateMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const [editingCollection, setEditingCollection] = useState<KnowledgeCollection | null>(null);
    const [isGenerateTestsModalOpen, setIsGenerateTestsModalOpen] = useState(false);
    const [generateTestsItems, setGenerateTestsItems] = useState<UnifiedItem[]>([]);
    const [isLinkToProjectModalOpen, setIsLinkToProjectModalOpen] = useState(false);
    const [linkToProjectItem, setLinkToProjectItem] = useState<UnifiedItem | null>(null);
    const [viewMode, setViewMode] = useState<'list' | 'dashboard'>('list');
    const createButtonRef = useRef<HTMLButtonElement>(null);
    const timeoutRef = useRef<NodeJS.Timeout | null>(null);

    const {
        // State
        editingId,
        editingType,
        title,
        content,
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
        isEditing,
        isLoading,
        isPending,
        fileInputRef,
        totalPages,

        // Setters
        setTitle,
        setContent,
        setTypeFilter,
        setDateFilter,
        setStatusFilter,
        setFilePagination,
        setEditingId,

        // Handlers
        handleSort,
        handleSave,
        handleBulkDelete,
        handleBulkDownload,
        handleBulkReindex,
        handleReindexFailed,
        handleSelectAll,
        handleSelectRow,
        handleCreatePage,
        handleUploadFile,
        handleEdit,
        handleDelete,
    } = useKnowledgeBase(searchTerm, selectedCollectionId);

    // Drag and drop
    const { isDragging: isDragActive, handleDragEnter, handleDragLeave, handleDragOver, handleDrop } = useDragAndDrop({
        onDropFiles: uploadFilesAsync
    });

    // Sync drag state with store
    useEffect(() => {
        const { setIsDragging } = useFileManagerStore.getState();
        setIsDragging(isDragActive);
    }, [isDragActive]);

    // File input handler
    const handleFileInputChange = useCallback((e: React.ChangeEvent<HTMLInputElement>) => {
        if (e.target.files && e.target.files.length > 0) {
            uploadFilesAsync(Array.from(e.target.files));
            e.target.value = '';
        }
    }, [uploadFilesAsync]);

    // View file handler
    const handleView = useCallback((item: UnifiedItem) => {
        if (item.type === 'file') {
            setViewingFile(item.originalItem as FileDto);
        }
    }, []);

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

    // Create menu handlers
    const updateMenuPosition = () => {
        if (createButtonRef.current) {
            const rect = createButtonRef.current.getBoundingClientRect();
            setMenuPosition({
                top: rect.bottom + 4,
                left: rect.right - 180
            });
        }
    };

    const handleCreateMouseEnter = () => {
        if (timeoutRef.current) {
            clearTimeout(timeoutRef.current);
            timeoutRef.current = null;
        }
        updateMenuPosition();
        setIsCreateMenuOpen(true);
    };

    const handleCreateMouseLeave = () => {
        timeoutRef.current = setTimeout(() => {
            setIsCreateMenuOpen(false);
        }, 150);
    };

    useEffect(() => {
        return () => {
            if (timeoutRef.current) {
                clearTimeout(timeoutRef.current);
            }
        };
    }, []);

    // Search handler
    const handleSearchChange = (value: string) => {
        setSearchTerm(value);
    };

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

    // Editor mode
    if (isEditing) {
        return (
            <ItemEditor
                title={title}
                content={content}
                isEditingFile={editingType === 'file'}
                isPending={isPending}
                onTitleChange={setTitle}
                onContentChange={setContent}
                onSave={handleSave}
                onCancel={() => setEditingId(null)}
            />
        );
    }

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    const createDropdownMenu = isCreateMenuOpen ? (
        <div
            className={styles.dropdownMenu}
            style={{
                position: 'fixed',
                top: menuPosition.top,
                left: menuPosition.left,
                zIndex: 9999
            }}
            onMouseEnter={handleCreateMouseEnter}
            onMouseLeave={handleCreateMouseLeave}
        >
            <button
                className={styles.dropdownItem}
                onClick={handleUploadFile}
            >
                <Upload size={16} />
                <span>Загрузить файлы</span>
            </button>
        </div>
    ) : null;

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

                    <div className={sharedStyles.contentInner}>
                        {/* Page Header */}
                        <SectionHeader
                            isPageHeader
                            title={<Heading level={2}>База знаний</Heading>}
                            actions={
                                <>
                                    {/* Toggle View Mode */}
                                    <button
                                        className={viewMode === 'dashboard' ? sharedStyles.primaryButton : sharedStyles.secondaryButton}
                                        onClick={() => setViewMode(viewMode === 'list' ? 'dashboard' : 'list')}
                                        title={viewMode === 'list' ? 'Показать дашборд покрытия' : 'Показать список'}
                                        style={{ display: 'flex', alignItems: 'center', gap: '6px' }}
                                    >
                                        <BarChart3 size={18} />
                                        <span>{viewMode === 'list' ? 'Аналитика' : 'Список'}</span>
                                    </button>
                                    {/* SearchInput */}
                                    <SearchInput
                                        value={searchTerm}
                                        onChange={handleSearchChange}
                                        placeholder="Поиск по базе знаний..."
                                        isAlwaysHighlighted={!!searchTerm}
                                    />
                                    {/* Кнопка Создать документ с меню при наведении */}
                                    <div style={{ position: 'relative', display: 'inline-flex' }}>
                                        <button
                                            ref={createButtonRef}
                                            className={sharedStyles.primaryButton}
                                            onClick={handleCreatePage}
                                            onMouseEnter={handleCreateMouseEnter}
                                            onMouseLeave={handleCreateMouseLeave}
                                        >
                                            <span>Создать документ</span>
                                        </button>
                                    </div>
                                </>
                            }
                        />

                        {/* Coverage Dashboard View */}
                        {viewMode === 'dashboard' ? (
                            <KnowledgeCoverageDashboard />
                        ) : (
                        <>
                        <FilterBar
                            typeFilter={typeFilter}
                            dateFilter={dateFilter}
                            statusFilter={statusFilter}
                            selectedCount={selectedIds.size}
                            hasSelectedFailed={hasSelectedFailed}
                            onTypeFilterChange={setTypeFilter}
                            onDateFilterChange={setDateFilter}
                            onStatusFilterChange={setStatusFilter}
                            onBulkDownload={onBulkDownload}
                            onBulkReindex={onBulkReindex}
                            onReindexFailed={onReindexFailed}
                            onBulkDelete={onBulkDelete}
                            onBulkGenerateTests={handleBulkGenerateTests}
                            onOpenConfig={() => setIsConfigOpen(true)}
                        />

                        <DataGrid
                            items={filteredAndSortedItems}
                            selectedIds={selectedIds}
                            sortBy={sortBy}
                            sortDirection={sortDirection}
                            isLoading={isLoading}
                            searchTerm={searchTerm}
                            onSort={handleSort}
                            onSelectAll={handleSelectAll}
                            onSelectRow={handleSelectRow}
                            onEdit={handleEdit}
                            onView={handleView}
                            onDelete={handleDelete}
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
                                // Refresh the file list after linking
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

                        <StatsFooter
                            totalSize={stats.totalSize}
                            totalPages={stats.totalPages}
                            totalFiles={stats.totalFiles}
                            indexedCount={stats.indexedCount}
                            errorCount={stats.errorCount}
                        />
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

                    {createDropdownMenu && ReactDOM.createPortal(createDropdownMenu, document.body)}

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
