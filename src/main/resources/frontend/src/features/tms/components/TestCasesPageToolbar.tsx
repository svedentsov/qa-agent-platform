import React, { FC } from 'react';
import { Plus } from 'lucide-react';
import { SearchInput } from '../../../components/SearchInput';
import { useTestCasesStore } from '../useTestCasesStore';
import { Heading } from '../../../components/elements';
import styles from './TestCasesPageToolbar.module.css';

interface TestCasesPageToolbarProps {
  onCreateProject: () => void;
}

export const TestCasesPageToolbar: FC<TestCasesPageToolbarProps> = ({ onCreateProject }) => {
  const { searchTerm, setSearchTerm } = useTestCasesStore();

  return (
    <div className={styles.toolbar} role="toolbar">
      <Heading level={1} className={styles.pageTitle}>Тест-кейсы</Heading>

      <div className={styles.rightActions}>
        <div className={styles.searchWrapper}>
          <SearchInput
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Найти проект..."
            isAlwaysHighlighted={!!searchTerm}
          />
        </div>

        <button
          className={styles.addButton}
          onClick={onCreateProject}
          aria-label="Создать новый проект"
        >
          <Plus size={16} />
          <span>Новый проект</span>
        </button>
      </div>
    </div>
  );
};
