import React, { FC } from 'react';
import { Plus } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import { SearchInput } from '../../../components/SearchInput';
import { useIntegrationsStore } from '../useIntegrationsStore';
import styles from './IntegrationsPageToolbar.module.css';

export const IntegrationsPageToolbar: FC = () => {
    const { navigate, pathname } = useRouter();
    const { searchTerm, setSearchTerm } = useIntegrationsStore();
    const isEditMode = pathname.startsWith('/integrations/edit/');
    if (isEditMode) return null;

    return (
        <div className={styles.toolbar}>
            <div className={styles.searchWrapper}>
                <SearchInput
                    value={searchTerm}
                    onChange={setSearchTerm}
                    placeholder="Найти интеграцию..."
                    isAlwaysHighlighted={!!searchTerm}
                />
            </div>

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
