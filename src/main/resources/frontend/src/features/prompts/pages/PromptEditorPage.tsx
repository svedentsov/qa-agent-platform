import React, { useEffect } from 'react';
import { Terminal } from 'lucide-react';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { usePromptStore } from '../usePromptStore';
import { PromptSidebar } from '../components/PromptSidebar';
import { PromptWorkspace } from '../components/PromptWorkspace';
import { SectionHeader, SearchInput, Heading } from '../../../components';
import sharedStyles from '../styles/shared.module.css';
import styles from './PromptEditorPage.module.css';

export const PromptEditorPage = () => {
    const setTitle = usePageTitleStore(s => s.setTitle);
    const { activeTabId, searchTerm, setSearchTerm } = usePromptStore();

    useEffect(() => {
        setTitle('Редактор шаблонов');
        return () => { setTitle(null); };
    }, [setTitle]);

    return (
        <div className={styles.pageContainer}>
            <SectionHeader
                isPageHeader
                title={<Heading level={2}>Шаблоны</Heading>}
                actions={
                    <SearchInput 
                        value={searchTerm} 
                        onChange={setSearchTerm} 
                        placeholder="Поиск..." 
                        size="small"
                    />
                }
            />
            <div className={styles.mainContent}>
                <PromptSidebar />
                <div className={styles.workspace}>
                    {activeTabId ? (
                        <PromptWorkspace />
                    ) : (
                        <div className={sharedStyles.emptyState}>
                            <Terminal size={48} strokeWidth={1} />
                            <p>Выберите системный шаблон для редактирования</p>
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};
