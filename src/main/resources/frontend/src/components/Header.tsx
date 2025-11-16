import React, { FC } from 'react';
import { usePageTitleStore } from '../state/usePageTitleStore';
import styles from './Header.module.css';

/**
 * @interface HeaderProps
 * @description Пропсы для компонента Header.
 */
interface HeaderProps {
  /** @param {FC | null} Toolbar - Компонент панели инструментов, может быть null. */
  Toolbar: FC | null;
}

/**
 * Глобальный компонент заголовка приложения.
 * Отображает заголовок и панель инструментов, специфичную для текущей страницы.
 * Теперь является полностью "глупым" компонентом, получая заголовок из глобального стора.
 * @param {HeaderProps} props - Пропсы компонента.
 * @returns {React.ReactElement | null}
 */
export const Header: FC<HeaderProps> = ({ Toolbar }) => {
    const title = usePageTitleStore(state => state.title);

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
