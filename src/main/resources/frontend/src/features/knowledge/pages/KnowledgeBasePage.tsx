import React, { FC, useEffect, useState, useCallback, useRef } from 'react';
import { UploadCloud, Download, RefreshCw, AlertTriangle, Trash, Play, Settings, Upload } from 'lucide-react';
import * as ReactDOM from 'react-dom';
import { useThemeStore } from '../../../state/useThemeStore';
import { useFileManagerStore } from '../hooks/useFileManagerStore';
import { useFileUpload } from '../hooks/useFileUpload';
import { useKnowledgeBase } from '../hooks/useKnowledgeBase';
import { useDragAndDrop } from '../../../hooks/useDragAndDrop';
import { SearchInput, SectionHeader, Heading, Button } from '../../../components';
import { KnowledgeConfigPanel } from '../components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../components/FileUploadProgress';
import { PaginationControls } from '../components/PaginationControls';
import { FileViewerModal } from '../components/FileViewerModal';
import { ItemEditor } from '../components/ItemEditor';
import { DataTableToolbar, BulkActionButton, TableToolbarButton } from '../../../components/table-toolbar';
import { TypeFilter, DateFilter } from '../types';
import { KnowledgeDataTable } from '../components/KnowledgeDataTable';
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
                                {/* SearchInput */}
                                <SearchInput
                                    value={searchTerm}
                                    onChange={handleSearchChange}
                                    placeholder="Поиск по базе знаний..."
                                    isAlwaysHighlighted={!!searchTerm}
                                />
                                {/* Кнопка Создать документ с меню при наведении */}
                                <div style={{ position: 'relative', display: 'inline-flex' }}>
                                    <Button
                                        ref={createButtonRef}
                                        variant="black"
                                        onClick={handleCreatePage}
                                        onMouseEnter={handleCreateMouseEnter}
                                        onMouseLeave={handleCreateMouseLeave}
                                    >
                                        Создать документ
                                    </Button>
                                </div>
                            </>
                        }
                    />

                    <div className={sharedStyles.contentInner}>
                        {/* Coverage Dashboard View */}
                        {viewMode === 'dashboard' ? (
                            <KnowledgeCoverageDashboard />
                        ) : (
                        <>
                        {/* Toolbar with bulk actions - like TestCasesPage */}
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
                                    <TableToolbarButton
                                        icon={<AlertTriangle size={18} />}
                                        variant="warning"
                                        active={hasSelectedFailed}
                                        tooltip="Переиндексировать записи с ошибками"
                                        onClick={onReindexFailed}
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
                                    {/* Фильтры */}
                                    <select 
                                        className={styles.filterSelect} 
                                        value={typeFilter} 
                                        onChange={(e) => setTypeFilter(e.target.value as TypeFilter)}
                                    >
                                        <option value="ALL">Все типы</option>
                                        <option value="page">Страницы</option>
                                        <option value="file">Файлы</option>
                                    </select>
                                    <select 
                                        className={styles.filterSelect} 
                                        value={dateFilter} 
                                        onChange={(e) => setDateFilter(e.target.value as DateFilter)}
                                    >
                                        <option value="ALL">За все время</option>
                                        <option value="today">Сегодня</option>
                                        <option value="7days">За последние 7 дней</option>
                                        <option value="30days">За последние 30 дней</option>
                                    </select>
                                    <select 
                                        className={styles.filterSelect} 
                                        value={statusFilter} 
                                        onChange={(e) => setStatusFilter(e.target.value)}
                                    >
                                        <option value="ALL">Все статусы</option>
                                        <option value="SUCCESS">Готов</option>
                                        <option value="INDEXING">Индексация</option>
                                        <option value="FAILED">Ошибка</option>
                                        <option value="PENDING">Ожидание</option>
                                    </select>
                                </>
                            }
                            right={
                                <TableToolbarButton
                                    icon={<Settings size={18} />}
                                    iconOnly={false}
                                    onClick={() => setIsConfigOpen(true)}
                                >
                                    Конфигурация
                                </TableToolbarButton>
                            }
                        />

                        <div className={styles.tableWrapper}>
                            <KnowledgeDataTable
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
