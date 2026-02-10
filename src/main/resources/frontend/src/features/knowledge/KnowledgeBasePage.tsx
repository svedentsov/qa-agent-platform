import React, { FC, useEffect, useState, useCallback } from 'react';
import { UploadCloud } from 'lucide-react';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useFileManagerStore } from './hooks/useFileManagerStore';
import { useFileUpload } from './hooks/useFileUpload';
import { useKnowledgeBase } from './hooks/useKnowledgeBase';
import { useDragAndDrop } from '../../hooks/useDragAndDrop';
import { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
import { KnowledgeConfigPanel } from './components/KnowledgeConfigPanel';
import { FileUploadProgress } from './components/FileUploadProgress';
import { PaginationControls } from './components/PaginationControls';
import { FileViewerModal } from './components/FileViewerModal';
import { ItemEditor } from './components/ItemEditor';
import { FilterBar } from './components/FilterBar';
import { DataGrid } from './components/DataGrid';
import { StatsFooter } from './components/StatsFooter';
import { UnifiedItem } from './types';
import { FileDto } from '../../types';
import styles from './KnowledgeBase.module.css';
import fileManagerStyles from './FileManager.module.css';

export const KnowledgeBasePage: FC = () => {
    const { searchTerm } = useFileManagerStore();
    const setPageTitle = usePageTitleStore(s => s.setTitle);
    const setToolbar = usePageTitleStore(s => s.setToolbar);
    const contentLayout = useThemeStore(s => s.contentLayout);

    const { uploads, uploadFilesAsync } = useFileUpload();
    const [isConfigOpen, setIsConfigOpen] = useState(false);
    const [viewingFile, setViewingFile] = useState<FileDto | null>(null);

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
    } = useKnowledgeBase(searchTerm);

    // Drag and drop
    const { isDragging: isDragActive, handleDragEnter, handleDragLeave, handleDragOver, handleDrop } = useDragAndDrop({
        onDropFiles: uploadFilesAsync
    });

    // Sync drag state with store
    useEffect(() => {
        const { setIsDragging } = useFileManagerStore.getState();
        setIsDragging(isDragActive);
    }, [isDragActive]);

    // Set page title and toolbar
    useEffect(() => {
        if (!isEditing) {
            setPageTitle('База знаний');
            setToolbar(
                <KnowledgePageToolbar
                    onCreatePage={handleCreatePage}
                    onUploadFile={handleUploadFile}
                />
            );
        } else {
            setPageTitle(null);
            setToolbar(null);
        }
        return () => {
            setToolbar(null);
            setPageTitle(null);
        };
    }, [isEditing, setPageTitle, setToolbar, handleCreatePage, handleUploadFile]);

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

    const containerClass = `${styles.pageContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;

    return (
        <div
            className={containerClass}
            onDragEnter={handleDragEnter}
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
        >
            {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

            {isDragActive && (
                <div className={fileManagerStyles.dragOverlay} style={{
                    position: 'absolute',
                    top: 0, left: 0, right: 0, bottom: 0,
                    backgroundColor: 'hsl(var(--primary) / 0.1)',
                    border: '2px dashed hsl(var(--primary))',
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    zIndex: 100,
                    pointerEvents: 'none'
                }}>
                    <UploadCloud size={48} style={{ color: 'hsl(var(--primary))', marginBottom: '1rem' }} />
                    <span style={{ color: 'hsl(var(--primary))', fontSize: '1.2rem' }}>Отпустите файлы для загрузки</span>
                </div>
            )}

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
    );
};
