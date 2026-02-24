import React, { FC, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Terminal } from 'lucide-react';
import { usePromptStore } from '../usePromptStore';
import * as promptApi from '../api/promptApi';
import { SectionHeader } from '../../../components';
import { EditorToolbar } from './EditorToolbar';
import { CodeEditor } from './CodeEditor';
import { DiffViewer } from './DiffViewer';
import sharedStyles from '../styles/shared.module.css';
import styles from './PromptWorkspace.module.css';

export const PromptWorkspace: FC = () => {
    const { activeTabId, tabs, updateActiveTabContent, markActiveTabSaved } = usePromptStore();
    const activeTab = tabs.find(t => t.id === activeTabId);

    const [showDiff, setShowDiff] = useState(false);
    const [isCopied, setIsCopied] = useState(false);
    const queryClient = useQueryClient();

    const saveMutation = useMutation({
        mutationFn: () => promptApi.savePrompt(activeTabId!, activeTab!.content),
        onSuccess: () => {
            toast.success('Сохранено');
            markActiveTabSaved();
            queryClient.invalidateQueries({ queryKey: ['prompt', activeTabId] });
        },
        onError: (e) => toast.error(`Ошибка: ${e.message}`)
    });

    const resetMutation = useMutation({
        mutationFn: () => promptApi.resetPrompt(activeTabId!),
        onSuccess: async () => {
            toast.success('Сброшено');
            await queryClient.invalidateQueries({ queryKey: ['prompt', activeTabId] });
            const content = await queryClient.fetchQuery({
                queryKey: ['prompt', activeTabId],
                queryFn: () => promptApi.getPromptContent(activeTabId!)
            });
            updateActiveTabContent(content);
            markActiveTabSaved();
        }
    });

    const handleCopy = () => {
        navigator.clipboard.writeText(activeTab?.content || '');
        setIsCopied(true);
        setTimeout(() => setIsCopied(false), 2000);
    };

    if (!activeTab) {
        return (
            <div className={sharedStyles.emptyState}>
                <Terminal size={48} strokeWidth={1} />
                <p>Выберите шаблон для редактирования</p>
            </div>
        );
    }

    return (
        <div className={styles.workspace}>
            <EditorToolbar
                onSave={() => saveMutation.mutate()}
                onReset={() => { if(confirm('Сбросить?')) resetMutation.mutate(); }}
                onCopy={handleCopy}
                isSaving={saveMutation.isPending}
                isResetting={resetMutation.isPending}
                showDiff={showDiff}
                onToggleDiff={() => setShowDiff(!showDiff)}
                isCopied={isCopied}
            />

            <div className={styles.contentArea}>
                {showDiff ? (
                    <DiffViewer
                        original={activeTab.originalContent}
                        modified={activeTab.content}
                        onModifiedChange={updateActiveTabContent}
                    />
                ) : (
                    <CodeEditor
                        content={activeTab.content}
                        onChange={updateActiveTabContent}
                    />
                )}
            </div>
        </div>
    );
};
