import React, { useState, useEffect, useRef } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { ProjectDashboard } from './ProjectDashboard';
import { TestCasesList } from './TestCasesList';
import { SourcesTab } from './SourcesTab';
import { TestRunsTab } from './TestRunsTab';
import { TestPlansTab } from './TestPlansTab';
import { ImportSourceModal } from './ImportSourceModal';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { useRouter } from '../../../hooks/useRouter';
import { Heading, SectionHeader } from '../../../components';
import styles from './ProjectTestCasesContent.module.css';

interface ProjectTestCasesContentProps {
    projectId: string;
    onEditTestCase?: (testCaseId: string) => void;
    onCreateTestCase?: () => void;
}

type TabType = 'list' | 'runs' | 'plans' | 'reports' | 'sources';

export const ProjectTestCasesContent: React.FC<ProjectTestCasesContentProps> = ({
    projectId,
    onCreateTestCase
}) => {
    const tabsRef = useRef<HTMLDivElement>(null);
    const { pathname, search, navigate } = useRouter();
    
    // Callbacks for header actions from child components
    const [onCreatePlan, setOnCreatePlan] = useState<(() => void) | null>(null);
    const [onCreateRun, setOnCreateRun] = useState<(() => void) | null>(null);
    const [isImportModalOpen, setIsImportModalOpen] = useState(false);
    
    // Get initial tab from URL - defaults to 'list'
    const getInitialTab = (): TabType => {
        const params = new URLSearchParams(window.location.search);
        const tab = params.get('tab');
        if (tab === 'runs') return 'runs';
        if (tab === 'plans') return 'plans';
        if (tab === 'reports') return 'reports';
        if (tab === 'sources') return 'sources';
        return 'list';
    };
    
    const [activeTab, setActiveTab] = useState<TabType>(getInitialTab);
    const [highlightKey, setHighlightKey] = useState(0);
    
    // Use sliding highlight for tabs - recalculate when project or tab changes
    const highlightStyle = useSlidingHighlight(tabsRef, activeTab, { direction: 'horizontal' }, [projectId, highlightKey]);
    
    // Update URL when tab changes
    const handleTabChange = (tab: TabType) => {
        setActiveTab(tab);
        setHighlightKey(prev => prev + 1);
        const newUrl = `${pathname}?tab=${tab}`;
        window.history.replaceState({ pathname, tab }, '', newUrl);
    };
    
    // Ensure URL has tab parameter on first load (defaults to list)
    useEffect(() => {
        const params = new URLSearchParams(search);
        if (!params.has('tab')) {
            const newUrl = `${pathname}?tab=list`;
            window.history.replaceState({ pathname, tab: 'list' }, '', newUrl);
        }
    }, [pathname, search]);
    
    // Sync tab with URL when projectId changes (project switch)
    useEffect(() => {
        // When project changes, read tab from URL and update state
        const params = new URLSearchParams(search);
        const tabFromUrl = params.get('tab');
        
        let newTab: TabType = 'list';
        if (tabFromUrl === 'runs') newTab = 'runs';
        else if (tabFromUrl === 'plans') newTab = 'plans';
        else if (tabFromUrl === 'reports') newTab = 'reports';
        else if (tabFromUrl === 'sources') newTab = 'sources';
        
        setActiveTab(newTab);
        setHighlightKey(prev => prev + 1);
    }, [projectId]); // Only trigger on projectId change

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

    // Функция для получения заголовка actions в зависимости от таба
    const getActionsForTab = () => {
        if (activeTab === 'list') {
            return (
                <button
                    className={styles.primaryBlackBtn}
                    onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/tms/new?projectId=${projectId}`)}
                >
                    Создать тест-кейс
                </button>
            );
        }
        if (activeTab === 'plans' && onCreatePlan) {
            return (
                <button
                    className={styles.primaryBlackBtn}
                    onClick={onCreatePlan}
                >
                    Создать план
                </button>
            );
        }
        if (activeTab === 'runs' && onCreateRun) {
            return (
                <button
                    className={styles.primaryBlackBtn}
                    onClick={onCreateRun}
                >
                    Создать прогон
                </button>
            );
        }
        if (activeTab === 'sources') {
            return (
                <button
                    className={styles.primaryBlackBtn}
                    onClick={() => setIsImportModalOpen(true)}
                >
                    Импортировать источник
                </button>
            );
        }
        return null;
    };

    return (
        <div className={styles.container}>
            {/* Page Header */}
            <SectionHeader
                isPageHeader
                title={<><Heading level={2} className={styles.pageTitle}>Тестирование</Heading></>}
                actions={getActionsForTab()}
            >
                <div ref={tabsRef} className={styles.tabs}>
                    <div className={styles.tabsHighlight} style={highlightStyle} aria-hidden="true" />
                    <button
                        data-highlight-id="list"
                        className={`${styles.tab} ${activeTab === 'list' ? styles.tabActive : ''}`}
                        onClick={() => handleTabChange('list')}
                    >
                        Тест-кейсы
                    </button>
                    <button
                        data-highlight-id="runs"
                        className={`${styles.tab} ${activeTab === 'runs' ? styles.tabActive : ''}`}
                        onClick={() => handleTabChange('runs')}
                    >
                        Тестовые прогоны
                    </button>
                    <button
                        data-highlight-id="plans"
                        className={`${styles.tab} ${activeTab === 'plans' ? styles.tabActive : ''}`}
                        onClick={() => handleTabChange('plans')}
                    >
                        Планы тестирования
                    </button>
                    <button
                        data-highlight-id="sources"
                        className={`${styles.tab} ${activeTab === 'sources' ? styles.tabActive : ''}`}
                        onClick={() => handleTabChange('sources')}
                    >
                        Источники
                    </button>
                    <button
                        data-highlight-id="reports"
                        className={`${styles.tab} ${activeTab === 'reports' ? styles.tabActive : ''}`}
                        onClick={() => handleTabChange('reports')}
                    >
                        Отчёты
                    </button>
                </div>
            </SectionHeader>

            {/* Content based on active tab */}
            <div className={styles.content} key={`${projectId}-${activeTab}`}>
                {activeTab === 'list' && <TestCasesList projectId={projectId} onCreateTestCase={onCreateTestCase} />}
                {activeTab === 'runs' && <TestRunsTab projectId={projectId} onRegisterCreateAction={(action) => setOnCreateRun(() => action)} />}
                {activeTab === 'plans' && <TestPlansTab projectId={projectId} onRegisterCreateAction={(action) => setOnCreatePlan(() => action)} />}
                {activeTab === 'reports' && <ProjectDashboard testCases={testCases} />}
                {activeTab === 'sources' && <SourcesTab key={`sources-${projectId}`} projectId={projectId} />}
            </div>

            {/* Import Source Modal */}
            <ImportSourceModal
                isOpen={isImportModalOpen}
                onClose={() => setIsImportModalOpen(false)}
                projectId={projectId}
            />
        </div>
    );
};