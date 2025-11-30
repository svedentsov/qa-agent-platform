import React, { FC } from 'react';
import { Bot } from 'lucide-react'; // Используем иконку робота как логотип
import styles from './SidebarHeader.module.css';

/**
 * Компонент заголовка боковой панели.
 * Отображает название продукта и его версию.
 */
export const SidebarHeader: FC = () => {
    return (
        <div className={styles.headerContainer}>
            <div className={styles.headerContent}>
                <div className={styles.logoBox}>
                    <Bot className={styles.logoIcon} />
                </div>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>QA RAG Платформа</span>
                    <span className={styles.projectPlan}>v1.0.0 Beta</span>
                </div>
            </div>
        </div>
    );
};
