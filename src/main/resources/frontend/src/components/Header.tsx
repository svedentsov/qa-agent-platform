import React, { FC } from 'react';
import { usePageTitleStore } from '../state/usePageTitleStore';
import styles from './Header.module.css';

interface HeaderProps {
  DefaultToolbar: FC | null;
}

export const Header: FC<HeaderProps> = ({ DefaultToolbar }) => {
    const title = usePageTitleStore(state => state.title);
    const CustomToolbar = usePageTitleStore(state => state.toolbarComponent);
    if (CustomToolbar) {
        return (
            <header className={styles.header}>
                <div className={styles.headerContent} style={{ width: '100%' }}>
                    {CustomToolbar}
                </div>
            </header>
        );
    }

    if (!title && !DefaultToolbar) {
        return null;
    }

    return (
        <header className={styles.header}>
            <div className={styles.headerContent}>
                {title && <h1 className={styles.title}>{title}</h1>}
            </div>
            <div className={styles.rightActions}>
                {DefaultToolbar && <DefaultToolbar />}
            </div>
        </header>
    );
};
