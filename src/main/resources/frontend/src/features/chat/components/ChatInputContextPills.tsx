import { FC } from 'react';
import { Bot, Book, FileText, Library, X } from 'lucide-react';
import styles from './ChatInput.module.css';

interface AttachedFile {
    id: string;
    fileName: string;
}

interface ChatInputContextPillsProps {
    attachedFiles: AttachedFile[];
    agentMentionCount: number;
    knowledgeMentionCount: number;
    promptUsageCount: number;
    onClearSelection: () => void;
}

const pluralRu = (count: number, one: string, few: string, many: string) => {
    const abs = Math.abs(count);
    const mod10 = abs % 10;
    const mod100 = abs % 100;
    if (mod10 === 1 && mod100 !== 11) {
        return one;
    }
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
        return few;
    }
    return many;
};

const countLabel = (count: number, one: string, few: string, many: string) =>
    `${count} ${pluralRu(count, one, few, many)}`;

export const ChatInputContextPills: FC<ChatInputContextPillsProps> = ({
    attachedFiles,
    agentMentionCount,
    knowledgeMentionCount,
    promptUsageCount,
    onClearSelection,
}) => (
    <div className={styles.contextPillsContainer} aria-label="Контекст запроса">
        {attachedFiles.map(file => (
            <div key={file.id} className={styles.filePill}>
                <FileText size={14} />
                <span className={styles.attachmentName}>{file.fileName}</span>
                <button type="button" className={styles.removeAttachmentButton} onClick={() => onClearSelection()}>
                    <X size={14}/>
                </button>
            </div>
        ))}
        {agentMentionCount > 0 && (
            <span className={styles.contextPill}>
                <Bot size={13} />
                {countLabel(agentMentionCount, 'агент', 'агента', 'агентов')}
            </span>
        )}
        {knowledgeMentionCount > 0 && (
            <span className={styles.contextPill}>
                <Book size={13} />
                {countLabel(knowledgeMentionCount, 'источник', 'источника', 'источников')}
            </span>
        )}
        {promptUsageCount > 0 && (
            <span className={styles.contextPill}>
                <Library size={13} />
                {countLabel(promptUsageCount, 'промпт', 'промпта', 'промптов')}
            </span>
        )}
    </div>
);
