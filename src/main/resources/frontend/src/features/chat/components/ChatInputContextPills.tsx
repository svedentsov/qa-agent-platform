import { FC } from 'react';
import { Bot, Book, FileText, Library, X } from 'lucide-react';
import styles from './ChatInput.module.css';

interface AttachedFile {
    id: string;
    fileName: string;
    source?: {
        sourceId: string;
        versionId: string;
        contentHash: string;
        status: string;
    } | null;
    sourceVersionNumber?: number | null;
}

interface ChatInputContextPillsProps {
    attachedFiles: AttachedFile[];
    agentMentionCount: number;
    knowledgeMentionCount: number;
    promptUsageCount: number;
    onRemoveFile: (fileId: string) => void;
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
    onRemoveFile,
}) => (
    <div className={styles.contextPillsContainer} aria-label="Контекст запроса">
        {attachedFiles.map(file => {
            const duplicateName = attachedFiles.some(candidate =>
                candidate.id !== file.id && candidate.fileName === file.fileName
            );
            const identitySuffix = duplicateName ? ` ID ${file.id.slice(0, 8)}` : '';
            return (
                <div
                    key={file.id}
                    className={styles.filePill}
                    data-testid={`chat-source-pill-${file.id}`}
                    data-source-id={file.source?.sourceId}
                    data-source-version-id={file.source?.versionId}
                    data-source-content-hash={file.source?.contentHash}
                    data-source-status={file.source?.status}
                    data-version-id={file.source?.versionId}
                    data-content-hash={file.source?.contentHash}
                    data-status={file.source?.status}
                >
                    <FileText size={14} />
                    <span className={styles.attachmentName}>{file.fileName}</span>
                    {file.source ? (
                        <span aria-label={`Статус источника ${file.source.status}`}>
                            {file.source.status} · v{file.sourceVersionNumber ?? '?'}{identitySuffix}
                        </span>
                    ) : duplicateName ? (
                        <span>{identitySuffix.trim()}</span>
                    ) : null}
                    <button
                        type="button"
                        className={styles.removeAttachmentButton}
                        aria-label={`Убрать файл ${file.fileName}${identitySuffix} из контекста`}
                        onClick={() => onRemoveFile(file.id)}
                    >
                        <X size={14}/>
                    </button>
                </div>
            );
        })}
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
