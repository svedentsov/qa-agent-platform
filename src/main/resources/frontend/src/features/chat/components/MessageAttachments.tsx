import React, { FC } from 'react';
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
        return `/knowledge/${encodeURIComponent(attachment.id)}`;
    }

    return `/knowledge/files/${encodeURIComponent(attachment.id)}`;
};

const openAttachmentInNewTab = (event: React.MouseEvent<HTMLAnchorElement>, attachment: Attachment) => {
    event.preventDefault();
    const openedWindow = window.open(getAttachmentHref(attachment), '_blank');
    if (openedWindow) {
        openedWindow.opener = null;
    }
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
                    onClick={(event) => openAttachmentInNewTab(event, at)}
                >
                    {at.type === 'FILE' ? <FileText className={styles.icon} /> : <Book className={styles.icon} />}
                    <span>{at.name}</span>
                </a>
            ))}
        </div>
    );
};
