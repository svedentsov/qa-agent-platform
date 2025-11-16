import React, { FC } from 'react';
import { useRouter } from '../hooks/useRouter';
import { useFilteredAgents } from '../features/agents/useAgentsPageStore';
import styles from './Header.module.css';

/**
 * @interface HeaderProps
 * @description Пропсы для компонента Header.
 */
interface HeaderProps {
  /** @param {string | null} title - Заголовок страницы, может быть null. */
  title: string | null;
  /** @param {FC | null} Toolbar - Компонент панели инструментов, может быть null. */
  Toolbar: FC | null;
}

/**
 * Глобальный компонент заголовка приложения.
 * Отображает заголовок и панель инструментов, специфичную для текущей страницы.
 * Логика заголовка для страницы агентов инкапсулирована внутри.
 * @param {HeaderProps} props - Пропсы компонента.
 * @returns {React.ReactElement | null}
 */
export const Header: FC<HeaderProps> = ({ title, Toolbar }) => {
    const { pathname } = useRouter();

    // ВЫЗЫВАЕМ ХУК БЕЗУСЛОВНО НА ВЕРХНЕМ УРОВНЕ
    // Это исправляет ошибку React Error #310.
    const { filteredCount, totalCount, isLevelFilterActive } = useFilteredAgents();

    let displayTitle = title;

    // Условную логику применяем к РЕЗУЛЬТАТАМ хуков, а не к их вызовам.
    if (pathname.startsWith('/agents') && title) {
        const countSuffix = isLevelFilterActive ? ` (${filteredCount}/${totalCount})` : ` (${totalCount})`;
        displayTitle = `${title}${countSuffix}`;
    }

    if (!displayTitle && !Toolbar) {
        return null;
    }

    return (
        <header className={styles.header}>
            <div className={styles.headerContent}>
                {displayTitle && <h1 className={styles.title}>{displayTitle}</h1>}
            </div>
            <div className={styles.rightActions}>
                {Toolbar && <Toolbar />}
            </div>
        </header>
    );
};
