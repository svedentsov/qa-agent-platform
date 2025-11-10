import React, { FC } from 'react';
import { useRouter } from '../hooks/useRouter';
import { AgentsPageToolbar } from '../features/agents/components/AgentsPageToolbar';
import { FileManagerHeaderToolbar } from '../features/file-manager/components/FileManagerHeaderToolbar';
import { useFilteredAgents } from '../features/agents/useAgentsPageStore';
import styles from './Header.module.css';

/**
 * @interface HeaderContent
 * @description Определяет, какой заголовок и тулбар отображать для текущего маршрута.
 */
interface HeaderContent {
  title: string | null;
  Toolbar: FC | null;
}

/**
 * Глобальный компонент заголовка приложения.
 * Отображает заголовок и панель инструментов, специфичную для текущей страницы.
 * Полностью декомпозирован и не содержит логики, специфичной для чата.
 * @returns {React.ReactElement}
 */
export const Header: FC = () => {
    const { pathname } = useRouter();
    // Хук useFilteredAgents вызывается здесь условно, так как он нужен только для страницы агентов.
    // Это демонстрирует, как данные могут быть получены на уровне заголовка.
    const { filteredCount, totalCount, isLevelFilterActive } = useFilteredAgents();

    const getHeaderContent = (path: string): HeaderContent => {
        if (path.startsWith('/files')) {
            return { title: 'Файловый менеджер', Toolbar: FileManagerHeaderToolbar };
        }
        if (path.startsWith('/agents')) {
            const countSuffix = isLevelFilterActive ? ` (${filteredCount}/${totalCount})` : '';
            return { title: `Каталог агентов${countSuffix}`, Toolbar: AgentsPageToolbar };
        }
        // Для всех остальных страниц, включая /docs, заголовок не отображается
        return { title: null, Toolbar: null };
    };

    const { title, Toolbar } = getHeaderContent(pathname);

    // Если для маршрута не нужен заголовок, компонент не рендерится.
    if (!title && !Toolbar) {
        return null;
    }

    return (
        <header className={styles.header}>
            <div className={styles.headerContent}>
                {title && <h1 className={styles.title}>{title}</h1>}
            </div>
            <div className={styles.rightActions}>
                {Toolbar && <Toolbar />}
            </div>
        </header>
    );
};
