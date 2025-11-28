import React, { useEffect, useRef, useMemo, useLayoutEffect, useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../../api';
import { AlertCircle } from 'lucide-react';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { usePromptStore } from './usePromptStore';
import { useDebounce } from '../../hooks/useDebounce';
import { TextHighlighter } from '../../components/TextHighlighter';
import { SearchInput } from '../../components/SearchInput';
import { PromptSummary } from '../../types';
import { PromptSidebar } from './components/PromptSidebar';
import { PromptWorkspace } from './components/PromptWorkspace';
import styles from './PromptEditorPage.module.css';

export const PromptEditorPage = () => {
    const setTitle = usePageTitleStore(s => s.setTitle);
    // Получаем saveMutation для использования внутри компонента, но логику вызова в eventListener сделаем иначе
    const { activeTabId, tabs } = usePromptStore();
    const activeTab = tabs.find(t => t.id === activeTabId);
    const content = activeTab?.content || '';

    useEffect(() => {
        setTitle(null);
        return () => { setTitle(null); };
    }, [setTitle]);

    // Логика сохранения через API
    const handleSave = async (id: string, text: string) => {
        try {
            await api.savePrompt(id, text);
            toast.success('Промпт сохранен!');
            usePromptStore.getState().markActiveTabSaved();
        } catch (e: any) {
            toast.error(`Ошибка сохранения: ${e.message}`);
        }
    };

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            // Ctrl+F для фокуса на поиске
            const isCtrlOrMeta = e.ctrlKey || e.metaKey;
            if (isCtrlOrMeta && (e.key.toLowerCase() === 'f' || e.key.toLowerCase() === 'а')) {
                e.preventDefault();
                const searchInput = document.querySelector('input[placeholder="Поиск шаблонов..."]') as HTMLInputElement;
                if (searchInput) searchInput.focus();
            }

            // Ctrl+S для сохранения
            if (isCtrlOrMeta && e.key.toLowerCase() === 's') {
                e.preventDefault();
                // Берем состояние напрямую из стора, чтобы избежать проблем с замыканиями
                const state = usePromptStore.getState();
                const currentTabId = state.activeTabId;
                const currentTab = state.tabs.find(t => t.id === currentTabId);

                if (currentTabId && currentTab && currentTab.isDirty) {
                    handleSave(currentTabId, currentTab.content);
                }
            }
        };
        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, []);

    return (
        <div className={styles.pageContainer}>
            <PromptSidebar />
            <PromptWorkspace />
        </div>
    );
};
