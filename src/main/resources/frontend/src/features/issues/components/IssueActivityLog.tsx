import React from 'react';
import { History } from 'lucide-react';
import styles from './IssueActivityLog.module.css';

interface IssueActivityLogProps {
    issueId: string;
}

export const IssueActivityLog: React.FC<IssueActivityLogProps> = () => {
    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <History size={18} />
                <h3 className={styles.title}>История изменений</h3>
            </div>

            <div className={styles.emptyState}>
                <History size={32} />
                <p>История изменений пока не ведется</p>
            </div>
        </div>
    );
};
