import React, { FC } from 'react';
import styles from '../KnowledgeBase.module.css';

interface StatsFooterProps {
    totalSize: string;
    totalPages: number;
    totalFiles: number;
    indexedCount: number;
    errorCount: number;
}

export const StatsFooter: FC<StatsFooterProps> = ({
    totalSize,
    totalPages,
    totalFiles,
    indexedCount,
    errorCount
}) => {
    return (
        <div className={styles.footer}>
            <span className={styles.footerItem}>Размер: {totalSize} KB</span>
            <div className={styles.footerRight}>
                <span className={styles.footerItem}>Страницы: {totalPages}</span>
                <span className={styles.footerItem}>Файлы: {totalFiles}</span>
                <span className={styles.footerItem}>Индексировано: {indexedCount}</span>
                <span className={styles.footerItem}>Ошибка: {errorCount}</span>
            </div>
        </div>
    );
};
