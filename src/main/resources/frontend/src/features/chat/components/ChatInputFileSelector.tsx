import { Dispatch, FC, RefObject, SetStateAction } from 'react';
import { Check, ChevronLeft, ChevronRight, FileText, Search } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import styles from './ChatInput.module.css';

type SourceSummary = {
    sourceId: string;
    versionId: string;
    contentHash: string;
    status: string;
};

interface RecentFile {
    id: string;
    fileName: string;
    source?: SourceSummary | null;
    sourceVersionNumber?: number | null;
}

interface ChatInputFileSelectorProps {
    fileSelectorRef: RefObject<HTMLDivElement>;
    isFileMenuOpen: boolean;
    setIsFileMenuOpen: Dispatch<SetStateAction<boolean>>;
    isLoading: boolean;
    recentFiles: RecentFile[];
    searchQuery: string;
    onSearchQueryChange: (query: string) => void;
    page: number;
    totalPages: number;
    onPageChange: (page: number) => void;
    selectedFileIds: Set<string>;
    onToggleFileSelection: (fileId: string) => void;
}

export const ChatInputFileSelector: FC<ChatInputFileSelectorProps> = ({
    fileSelectorRef,
    isFileMenuOpen,
    setIsFileMenuOpen,
    isLoading,
    recentFiles,
    searchQuery,
    onSearchQueryChange,
    page,
    totalPages,
    onPageChange,
    selectedFileIds,
    onToggleFileSelection,
}) => (
    <div
        ref={fileSelectorRef}
        className={styles.fileSelector}
        onClick={(event) => event.stopPropagation()}
    >
        <Tooltip content="Выбрать загруженный файл" position="top">
            <button
                type="button"
                className={`${styles.toolbarButton} ${isFileMenuOpen ? styles.toolbarButtonActive : ''}`}
                aria-label="Выбрать загруженный файл"
                title="Выбрать загруженный файл"
                aria-haspopup="menu"
                aria-expanded={isFileMenuOpen}
                data-testid="chat-source-picker"
                onClick={() => setIsFileMenuOpen(open => !open)}
                disabled={isLoading}
            >
                <FileText size={18} />
            </button>
        </Tooltip>
        {isFileMenuOpen && (
            <SelectionPopover align="start" size="md" role="menu" aria-label="Загруженные файлы">
                <label className={styles.fileSearchLabel}>
                    <Search size={14} aria-hidden="true" />
                    <span className={styles.srOnly}>Поиск загруженных файлов</span>
                    <input
                        type="search"
                        value={searchQuery}
                        onChange={(event) => onSearchQueryChange(event.target.value)}
                        placeholder="Найти файл"
                        aria-label="Поиск загруженных файлов"
                        data-testid="chat-source-search"
                    />
                </label>
                <div className={selectionPopoverStyles.list}>
                    {recentFiles.map(file => {
                        const selected = selectedFileIds.has(file.id);
                        const duplicateName = recentFiles.some(candidate =>
                            candidate.id !== file.id && candidate.fileName === file.fileName
                        );
                        return (
                            <button
                                key={file.id}
                                type="button"
                                className={`${selectionPopoverStyles.item} ${selected ? selectionPopoverStyles.itemActive : ''}`}
                                role="menuitemcheckbox"
                                aria-checked={selected}
                                data-testid={`chat-source-option-${file.id}`}
                                data-source-id={file.source?.sourceId}
                                data-source-version-id={file.source?.versionId}
                                data-source-content-hash={file.source?.contentHash}
                                data-source-status={file.source?.status}
                                data-version-id={file.source?.versionId}
                                data-content-hash={file.source?.contentHash}
                                data-status={file.source?.status}
                                onClick={() => onToggleFileSelection(file.id)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>{file.fileName}</span>
                                    <span className={selectionPopoverStyles.itemDescription}>
                                        {selected ? 'Прикреплено' : 'Прикрепить к сообщению'}
                                        {file.source && (
                                            <> · {file.source.status} · v{file.sourceVersionNumber ?? '?'}</>
                                        )}
                                        {duplicateName && <> · ID {file.id.slice(0, 8)}</>}
                                    </span>
                                </span>
                                {selected && <Check size={16} className={selectionPopoverStyles.itemCheck} />}
                            </button>
                        );
                    })}
                    {recentFiles.length === 0 && (
                        <div className={selectionPopoverStyles.status}>
                            {searchQuery ? 'Файлы не найдены' : 'Нет загруженных файлов'}
                        </div>
                    )}
                </div>
                {totalPages > 1 && (
                    <div className={styles.filePagination} aria-label="Страницы загруженных файлов">
                        <button
                            type="button"
                            aria-label="Предыдущая страница файлов"
                            disabled={page <= 0}
                            onClick={() => onPageChange(Math.max(0, page - 1))}
                        >
                            <ChevronLeft size={15} />
                        </button>
                        <span>Страница {page + 1} из {totalPages}</span>
                        <button
                            type="button"
                            aria-label="Следующая страница файлов"
                            disabled={page + 1 >= totalPages}
                            onClick={() => onPageChange(Math.min(totalPages - 1, page + 1))}
                        >
                            <ChevronRight size={15} />
                        </button>
                    </div>
                )}
            </SelectionPopover>
        )}
    </div>
);
