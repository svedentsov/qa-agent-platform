import React, { useEffect } from 'react';
import { Terminal, AlertCircle } from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { usePromptStore } from './usePromptStore';
import { PromptSidebar } from './components/PromptSidebar';
import { PromptWorkspace } from './components/PromptWorkspace';
import styles from './PromptEditorPage.module.css';

export const PromptEditorPage = () => {
    const setTitle = usePageTitleStore(s => s.setTitle);
    const { activeTabId } = usePromptStore();

    useEffect(() => {
        setTitle('Редактор шаблонов');
        return () => { setTitle(null); };
    }, [setTitle]);

    return (
        <div className={styles.pageContainer}>
            <PromptSidebar />
            <div style={{ flexGrow: 1, display: 'flex', flexDirection: 'column', minWidth: 0 }}>
                {activeTabId ? (
                    <PromptWorkspace />
                ) : (
                    <div style={{
                        display: 'flex',
                        flexDirection: 'column',
                        alignItems: 'center',
                        justifyContent: 'center',
                        height: '100%',
                        color: 'hsl(var(--muted-foreground))',
                        gap: '1rem'
                    }}>
                        <Terminal size={48} strokeWidth={1} />
                        <p>Выберите системный шаблон для редактирования</p>
                    </div>
                )}
            </div>
        </div>
    );
};
