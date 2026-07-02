import { FC } from 'react';
import styles from './PromptVariableDialog.module.css';

interface PromptPreviewProps {
    text: string;
}

export const PromptPreview: FC<PromptPreviewProps> = ({ text }) => (
    <div className={styles.preview}>
        <span className={styles.label}>Предпросмотр</span>
        <div className={styles.previewText}>{text}</div>
    </div>
);
