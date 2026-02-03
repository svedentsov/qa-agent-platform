import React, { FC } from 'react';
import { FileText, Book } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import styles from './MessageAttachments.module.css';

interface Attachment {
    id: string;
    name: string;
    type: 'FILE' | 'KNOWLEDGE';
}

interface MessageAttachmentsProps {
    attachments: Attachment[];
}

export const MessageAttachments: FC<MessageAttachmentsProps> = ({ attachments }) => {
    const { navigate } = useRouter();

    if (!attachments || attachments.length === 0) return null;

    const handleNavigate = (e: React.MouseEvent, attachment: Attachment) => {
        e.preventDefault();
        if (attachment.type === 'KNOWLEDGE') {
            navigate(`/knowledge?id=${attachment.id}`);
        } else {
            navigate(`/files?id=${attachment.id}`);
        }
    };

    return (
        <div className={styles.container}>
            {attachments.map((at, idx) => (
                <a
                    key={`${at.id}-${idx}`}
                    href="#"
                    className={styles.attachmentLink}
                    onClick={(e) => handleNavigate(e, at)}
                >
                    {at.type === 'FILE' ? <FileText className={styles.icon} /> : <Book className={styles.icon} />}
                    <span>{at.name}</span>
                </a>
            ))}
        </div>
    );
};
