import { Dispatch, FC, RefObject, SetStateAction } from 'react';
import { Check, FileText } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import styles from './ChatInput.module.css';

interface RecentFile {
    id: string;
    fileName: string;
}

interface ChatInputFileSelectorProps {
    fileSelectorRef: RefObject<HTMLDivElement>;
    isFileMenuOpen: boolean;
    setIsFileMenuOpen: Dispatch<SetStateAction<boolean>>;
    isLoading: boolean;
    recentFiles: RecentFile[];
    selectedFileIds: Set<string>;
    onToggleFileSelection: (fileId: string) => void;
}

export const ChatInputFileSelector: FC<ChatInputFileSelectorProps> = ({
    fileSelectorRef,
    isFileMenuOpen,
    setIsFileMenuOpen,
    isLoading,
    recentFiles,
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
                onClick={() => setIsFileMenuOpen(open => !open)}
                disabled={isLoading}
            >
                <FileText size={18} />
            </button>
        </Tooltip>
        {isFileMenuOpen && (
            <SelectionPopover align="start" size="md" role="menu" aria-label="Загруженные файлы">
                <div className={selectionPopoverStyles.list}>
                    {recentFiles.map(file => {
                        const selected = selectedFileIds.has(file.id);
                        return (
                            <button
                                key={file.id}
                                type="button"
                                className={`${selectionPopoverStyles.item} ${selected ? selectionPopoverStyles.itemActive : ''}`}
                                role="menuitemcheckbox"
                                aria-checked={selected}
                                onClick={() => onToggleFileSelection(file.id)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>{file.fileName}</span>
                                    <span className={selectionPopoverStyles.itemDescription}>
                                        {selected ? 'Прикреплено' : 'Прикрепить к сообщению'}
                                    </span>
                                </span>
                                {selected && <Check size={16} className={selectionPopoverStyles.itemCheck} />}
                            </button>
                        );
                    })}
                    {recentFiles.length === 0 && (
                        <div className={selectionPopoverStyles.status}>Нет загруженных файлов</div>
                    )}
                </div>
            </SelectionPopover>
        )}
    </div>
);
