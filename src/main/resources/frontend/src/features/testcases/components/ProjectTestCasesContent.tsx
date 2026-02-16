import React, { useState, useEffect, useCallback, useRef } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Plus, FileText, Loader2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { SourcesPanel } from './SourcesPanel';
import { ProjectDashboard } from './ProjectDashboard';
import { TestCasesList } from './TestCasesList';
import { useRouter } from '../../../hooks/useRouter';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import styles from './ProjectTestCasesContent.module.css';

interface ProjectTestCasesContentProps {
    projectId: string;
    onEditTestCase?: (testCaseId: string) => void;
    onCreateTestCase?: () => void;
}

export const ProjectTestCasesContent: React.FC<ProjectTestCasesContentProps> = ({
    projectId,
    onCreateTestCase
}) => {
    const { navigate, pathname } = useRouter();
    const queryClient = useQueryClient();
    const [showImportModal, setShowImportModal] = useState(false);
    const [showSourcesPanel, setShowSourcesPanel] = useState(false);
    const tabsRef = useRef<HTMLDivElement>(null);
    
    // Get initial tab from URL - defaults to 'list'
    const getInitialTab = () => {
        const params = new URLSearchParams(window.location.search);
        const tab = params.get('tab');
        return tab === 'stats' ? 'stats' : 'list';
    };
    
    const [activeTab, setActiveTab] = useState<'list' | 'stats'>(getInitialTab);
    const [highlightKey, setHighlightKey] = useState(0);
    
    // Use sliding highlight for tabs - recalculate when project or tab changes
    const highlightStyle = useSlidingHighlight(tabsRef, activeTab, { direction: 'horizontal' }, [projectId, highlightKey]);
    
    // Update URL when tab changes
    const handleTabChange = (tab: 'list' | 'stats') => {
        setActiveTab(tab);
        const newUrl = `${pathname}?tab=${tab}`;
        window.history.replaceState({ pathname, tab }, '', newUrl);
    };
    
    // Ensure URL has tab parameter on first load (defaults to list)
    useEffect(() => {
        const params = new URLSearchParams(window.location.search);
        if (!params.has('tab')) {
            const newUrl = `${pathname}?tab=list`;
            window.history.replaceState({ pathname, tab: 'list' }, '', newUrl);
        }
    }, [pathname]);
    
    // Listen for URL changes (back/forward buttons)
    useEffect(() => {
        const handlePopState = () => {
            const params = new URLSearchParams(window.location.search);
            const tab = params.get('tab');
            setActiveTab(tab === 'stats' ? 'stats' : 'list');
        };
        window.addEventListener('popstate', handlePopState);
        return () => window.removeEventListener('popstate', handlePopState);
    }, []);

    // Fetch project data
    const { data: project, isLoading: isProjectLoading } = useQuery({
        queryKey: ['testCaseProject', projectId],
        queryFn: () => api.getProject(projectId),
        enabled: !!projectId,
    });

    // Fetch test cases (needed for dashboard)
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    const handleImportFromConfluence = async (e: React.FormEvent<HTMLFormElement>) => {
        e.preventDefault();
        const formData = new FormData(e.currentTarget);

        try {
            await api.importFromConfluence({
                projectId,
                confluenceUrl: formData.get('confluenceUrl') as string,
                confluencePageId: formData.get('confluencePageId') as string || undefined,
                title: formData.get('title') as string || undefined
            });
            setShowImportModal(false);
            queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
            queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
        } catch (error) {
            console.error('Failed to import:', error);
        }
    };

    const isLoading = isProjectLoading || isTestCasesLoading;

    // Force recalculate highlight when loading completes or project changes
    useEffect(() => {
        if (!isLoading && tabsRef.current) {
            // Increment highlightKey to force recalculation of sliding highlight
            setHighlightKey(prev => prev + 1);
        }
    }, [isLoading, projectId]);

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <Loader2 className={styles.spinner} size={32} />
                <span>Загрузка...</span>
            </div>
        );
    }

    if (!project) {
        return (
            <div className={styles.emptyState}>
                <p>Проект не найден</p>
            </div>
        );
    }

    return (
        <div className={styles.container}>
            {/* Page Header */}
            <div className={styles.pageHeader}>
                <div className={styles.pageHeaderLeft}>
                    <h1 className={styles.pageTitle}>Тест-кейсы</h1>
                    <div ref={tabsRef} className={styles.tabs}>
                        <div className={styles.tabsHighlight} style={highlightStyle} aria-hidden="true" />
                        <button
                            data-highlight-id="list"
                            className={`${styles.tab} ${activeTab === 'list' ? styles.tabActive : ''}`}
                            onClick={() => handleTabChange('list')}
                        >
                            Список
                        </button>
                        <button
                            data-highlight-id="stats"
                            className={`${styles.tab} ${activeTab === 'stats' ? styles.tabActive : ''}`}
                            onClick={() => handleTabChange('stats')}
                        >
                            Статистика
                        </button>
                    </div>
                </div>
                <div className={styles.pageHeaderActions}>
                    <button
                        className={styles.secondaryBtn}
                        onClick={() => setShowSourcesPanel(true)}
                    >
                        <FileText size={16} />
                        Источники
                    </button>
                    <button
                        className={styles.primaryBtn}
                        onClick={() => setShowImportModal(true)}
                    >
                        Импорт из Confluence
                    </button>
                </div>
            </div>

            {/* Content based on active tab */}
            <div className={styles.content} key={`${projectId}-${activeTab}`}>
                {activeTab === 'stats' && <ProjectDashboard testCases={testCases} />}
                {activeTab === 'list' && <TestCasesList projectId={projectId} onCreateTestCase={onCreateTestCase} />}
            </div>

            {/* Import Modal */}
            {showImportModal && (
                <div className={styles.modalOverlay} onClick={() => setShowImportModal(false)}>
                    <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                        <h2>Импорт из Confluence</h2>
                        <form onSubmit={handleImportFromConfluence}>
                            <div className={styles.formGroup}>
                                <label htmlFor="title">Название</label>
                                <input
                                    type="text"
                                    id="title"
                                    name="title"
                                    placeholder="Например: User Story - Авторизация"
                                />
                            </div>
                            <div className={styles.formGroup}>
                                <label htmlFor="confluenceUrl">URL страницы *</label>
                                <input
                                    type="url"
                                    id="confluenceUrl"
                                    name="confluenceUrl"
                                    required
                                    placeholder="https://wiki.company.com/pages/viewpage.action?pageId=12345"
                                />
                            </div>
                            <div className={styles.formGroup}>
                                <label htmlFor="confluencePageId">Page ID</label>
                                <input
                                    type="text"
                                    id="confluencePageId"
                                    name="confluencePageId"
                                    placeholder="12345"
                                />
                            </div>
                            <div className={styles.modalActions}>
                                <button
                                    type="button"
                                    className={styles.secondaryBtn}
                                    onClick={() => setShowImportModal(false)}
                                >
                                    Отмена
                                </button>
                                <button type="submit" className={styles.primaryBtn}>
                                    Импортировать
                                </button>
                            </div>
                        </form>
                    </div>
                </div>
            )}

            {/* Sources Panel */}
            <SourcesPanel
                isOpen={showSourcesPanel}
                onClose={() => setShowSourcesPanel(false)}
                projectId={projectId}
            />
        </div>
    );
};
