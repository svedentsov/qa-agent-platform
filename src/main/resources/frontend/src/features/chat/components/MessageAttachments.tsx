import { FC } from 'react';
import { FileText, Book } from 'lucide-react';
import styles from './MessageAttachments.module.css';

interface Attachment {
    id: string;
    name: string;
    type: 'FILE' | 'KNOWLEDGE';
}

interface MessageAttachmentsProps {
    attachments: Attachment[];
}

export const getAttachmentHref = (attachment: Attachment): string => {
    if (attachment.type === 'KNOWLEDGE') {
        return `/knowledge/${encodeURIComponent(attachment.id)}?view=attachment`;
    }

    return `/knowledge/files/${encodeURIComponent(attachment.id)}?view=attachment`;
};

export const MessageAttachments: FC<MessageAttachmentsProps> = ({ attachments }) => {
    if (!attachments || attachments.length === 0) return null;

    return (
        <div className={styles.container}>
            {attachments.map((at, idx) => (
                <a
                    key={`${at.id}-${idx}`}
                    href={getAttachmentHref(at)}
                    target="_blank"
                    rel="noopener noreferrer"
                    className={styles.attachmentLink}
                >
                    {at.type === 'FILE' ? <FileText className={styles.icon} /> : <Book className={styles.icon} />}
                    <span>{at.name}</span>
                </a>
            ))}
        </div>
    );
};
