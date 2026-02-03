import React, { FC } from 'react';
import { Plus } from 'lucide-react';
import { SearchInput } from '../../../components/SearchInput';
import { useKnowledgeStore } from '../useKnowledgeStore';
import styles from './KnowledgePageToolbar.module.css';

interface KnowledgePageToolbarProps {
    onCreate: () => void;
}

export const KnowledgePageToolbar: FC<KnowledgePageToolbarProps> = ({ onCreate }) => {
    const { searchTerm, setSearchTerm } = useKnowledgeStore();

    return (
        <div className={styles.toolbar} role="toolbar">
            <h1 className={styles.pageTitle}>База знаний</h1>

            <div className={styles.rightActions}>
                <div className={styles.searchWrapper}>
                    <SearchInput
                        value={searchTerm}
                        onChange={setSearchTerm}
                        placeholder="Поиск по знаниям..."
                        isAlwaysHighlighted={!!searchTerm}
                    />
                </div>
                <button
                    className={styles.createBtn}
                    onClick={onCreate}
                    aria-label="Создать новую страницу знаний"
                >
                    <Plus size={18} />
                    <span>Создать страницу</span>
                </button>
            </div>
        </div>
    );
};
