import React, { FC } from 'react';
import { Plus } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import styles from './IntegrationsPageToolbar.module.css';

/**
 * Панель инструментов для страницы интеграций.
 * Отображается в глобальном хедере.
 */
export const IntegrationsPageToolbar: FC = () => {
    const { navigate, pathname } = useRouter();
    const isEditMode = pathname.startsWith('/integrations/edit/');
    if (isEditMode) {
        return null;
    }
    return (
        <div className={styles.toolbar}>
            <button
                className={styles.addButton}
                onClick={() => navigate('/integrations/add')}
                aria-label="Добавить новую интеграцию"
            >
                <Plus size={16} />
                <span>Добавить интеграцию</span>
            </button>
        </div>
    );
};
